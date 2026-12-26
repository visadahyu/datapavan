package org.visadahyu.datapavan.network.sensors

/**
 * Whether something held away from any call: outside it, and not within [SensorLog.NEAR_CALL_MS] of one, since Android silences a
 * recording as a call begins and may tell of either first. So it is sure only once no call began for that long.
 */
internal class Away(private var sure: Boolean = false, private var since: Long? = null) {
    fun seen(at: Long) {
        if (!sure && since == null) since = at
    }

    fun callBegan(from: Long) {
        if (SensorLog.near(since, from)) since = null else settle()
    }

    /** A call that begins from [from] on would be too late to be near it: when it was is held no longer than that. */
    fun settledBy(from: Long) {
        if (!SensorLog.near(since, from)) settle()
    }

    private fun settle() {
        sure = held
        since = null
    }

    /** With what held before it. */
    fun after(before: Away) = Away(sure || before.held, since)

    val held: Boolean get() = sure || since != null
}

/**
 * One of the phone's calls as "Now" goes by it (ADR 0060, decision 3), held as long as an edge may be its, or a use of "Now" lies
 * beside it. An edge is the call's until the careful end's margin, or [LATE_MS] after the early end where that is sooner: so an
 * app that holds a call's mode all night does not take the times from its night.
 */
internal class Called {
    /** When it began, or the ring that became it, for what Android's record tells beside it ([Naming]). */
    var from: Long? = null

    /** Its early end ([PhoneCall.overBy]), the next normal mode, and when the mode stopped being the phone's own, by the time since the phone started. */
    var early: Long? = null
    var ended: Long? = null
    var left: Long? = null

    /** From when on no edge is its, though no normal mode came. */
    val limit: Long? get() = early?.plus(LATE_MS)

    /** What may be its, the seconds before and after it among them; null once it is forgotten. */
    val span: CallSpan? get() = from?.let { CallSpan(it - SensorLog.NEAR_CALL_MS, listOfNotNull(limit, ended?.plus(SensorLog.NEAR_CALL_MS)).minOrNull()) }

    /** Whether it still goes on at [at]. */
    fun up(at: Long) = ended == null && limit.let { it == null || at < it }

    /** Whether an edge at [at] is its: [margin] after the normal mode at the latest. */
    fun touches(at: Long, margin: Long) = limit.let { it == null || at < it } && ended.let { it == null || at - it <= margin }

    /**
     * Whether its hour is over at [now]: from the first sign that the call was, and where none came, from when the mode was no more
     * the phone's.
     */
    fun forgotten(now: Long): Boolean = (early ?: ended ?: left)?.let { now - it >= HOUR_MS } == true

    /** When it was is held no more; that it is over, or was the phone's own no longer, is. The phone started long before ([HOUR_MS]). */
    fun forget() {
        from = null
        early = early?.let { 0 }
        ended = ended?.let { 0 }
        left = left?.let { 0 }
    }

    companion object {
        /** How long after a call's early end an edge is still taken for the call's. A choice, not a measurement. */
        const val LATE_MS = 10 * 60_000L

        /** How long after a call "Now" keeps the times of what the call touched (the maintainer, 2026-12-23). */
        const val HOUR_MS = 3_600_000L
    }
}

/**
 * One use of the microphone or of a camera as "Now" holds it (ADR 0060, decision 3): a recording or a camera in use, with the pieces
 * that follow it at once, by the history's own rule ([SensorLog.chains]). In memory alone.
 *
 * **Once a call's hour is over [forget] takes from it what would date the call,** for good and not only from the screen: an edge that
 * is the call's, with it the length; what the call changed, its silence and the order beside its own recording; and of an app that
 * is there for a piece begun in the call, that it was active then, since the connections say when an app was.
 */
internal class HeldUse private constructor(
    number: Long,
    val kind: SensorKind,
    val source: Int?,
    val camera: String?,
    val start: End,
    val end: End,
    pieces: Int?,
    private val parts: ArrayList<Part>,
    /** What Android's record tells of each piece, until it is told for good ([settle]); none of one that began with the mode off. */
    private val namings: ArrayList<Naming>,
) {
    /** One edge: its moment, null while it is still to come and once it is [gone]; and the call it lies in or beside. */
    class End(var at: Moment? = null, var by: Edge? = null, var call: Called? = null) {
        var gone = false
            private set

        fun forget(over: (Called) -> Boolean): Boolean {
            if (call?.let(over) != true) return false
            at = null
            by = null
            call = null
            gone = true
            return true
        }
    }

    /** A piece's question, for as long as its answer may still change; [call], where the piece began in a call or beside one. */
    class Part(val asked: Asked, var call: Called?) {
        /** Whether its call is an hour past and its apps are not told yet, the phone having slept: they come once it wakes, to [forget]. */
        var late = false
    }

    constructor(number: Long, kind: SensorKind, source: Int?, camera: String?, at: Moment, by: Edge, call: Called?, asked: Asked, naming: Naming? = null) :
        this(number, kind, source, camera, End(at, by, call), End(), 1, arrayListOf(Part(asked, call)), listOfNotNull(naming).toCollection(ArrayList(1))) {
        if (call != null) naming?.beganIn(call)
        if (naming == null) recordedOver.addUnread()
    }

    /**
     * Its place by its beginning, from 1 since the log began or was last cleared: the order of the uses held, and how a screen knows
     * one again. Once its beginning is forgotten it has another, below nought, which says nothing of what began before and after it.
     */
    var number = number
        private set

    /**
     * How many recordings, or times the camera was in use, it is made of; null for several once an edge is [End.gone]: a recorder's pieces
     * are as long as each other, so their number would tell how long it was.
     */
    var pieces = pieces
        private set

    /** The calls it ran in, each with whether that was under the phone's own mode, or under one any app can set, or both. */
    private val calls = LinkedHashMap<Called, Set<InCall>>()
    private var outside = false

    /** How long it had sound and silence; null once a call it ran in is forgotten, since the call silenced it. */
    private var heardMs: Long? = 0
    private var silencedMs: Long? = 0

    /**
     * What is told in its place then: how long it had silence, a call's time counted as what it had just before ([RanTogether]). Were nothing
     * told, its lack would tell of a call; and were the call's time left out, what is missing beside the line outside the app would.
     */
    private var silencedAwayMs = 0L

    /** Whether it began with the screen off, and how long it ran on with it off, up to [RAN_ON_MS]: more would tell when one began that a call did. */
    private var dark = start.at?.interactive == false
    private var offMs = 0L

    /** So much of both since its last piece ended: it is the use's once another piece goes on from it. */
    private var pausedSilencedMs = 0L
    private var pausedOffMs = 0L

    /** Whether the notice's number has it ([SensorLog.unlocked]): once for good. */
    var counted = false

    /** Whether the line has it though a call began it ([entersLine]): once for good. */
    var inLine = false

    /** From when on it counts though a call began or cut it, where its own edge does not say so ([countsFrom]). */
    private var later: Long? = null
    private var heard = Away()
    private var silent = Away()

    /**
     * The apps of the pieces whose answer is whole: of those begun away from any call, as the history would tell them; of the
     * others, with no reason that says when; and as "Now" shows them, where that is not the first of these alone.
     */
    private var away = Names()
    private var beside: Names? = null
    private var shown: Names? = null

    /** The record's answers for the pieces that are told for good; and whether a call it ran in is forgotten. */
    private val recordedOver = Told()
    private var callForgotten = false

    /**
     * What the record says of pieces, by all that was; of those begun away from any call as if there had been none, and of the others by their end; and of what a
     * call touched. **A piece that a call touched and that had no sound at all is left out of the last two** (the maintainer, 2026-12-26): from Android 12 on the
     * call silences a recorder, and the record holds no app for silence, so that it says nothing against the app of the other pieces.
     */
    private class Told {
        private val all = Answers()
        private val away = Answers()
        private val beside = Answers()
        private val touched = Answers()

        /** One was left out. */
        private var silent = false

        /** One began with the mode off: a name for the others is none for the whole. */
        fun addUnread() = listOf(all, away).forEach { it.add(null as Recorded?) }

        fun add(one: Naming) {
            all.add(one.now)
            if (!one.read) return away.add(null as Recorded?)
            val silenced = one.touched && one.now == Recorded.SILENT
            if (silenced) silent = true
            if (one.beganInCall) { if (!silenced) beside.add(one.kept ?: Recorded.UNSETTLED) } else one.kept?.let(away::add)
            if (one.touched && !silenced) touched.add(one.now)
        }

        fun add(other: Told) {
            all.add(other.all)
            away.add(other.away)
            beside.add(other.beside)
            touched.add(other.touched)
            silent = silent || other.silent
        }

        fun now(): Recorded? = all.whole

        /**
         * Once the call's hour is over. Of a use that has lost an [edge] to it, by all its pieces. Of one that has both, the answer of those the call did
         * not touch, only where each of the others that had sound had that same app alone: else a name would stand for a piece that has another or none
         * settled, and "for a part" would tell that something had happened. The words of one app speak of what had sound, with a call or without, so
         * that they tell of none.
         */
        fun kept(edge: Boolean): Recorded? {
            val touched = touched.whole
            if (edge) return Answers().also { it.add(away) }.also { it.add(beside) }.whole ?: Recorded.UNSETTLED.takeIf { touched != null || silent }
            val told = away.whole
            return if (touched == null || touched == told && touched.answer == Recorded.Answer.ONE) told ?: Recorded.UNSETTLED.takeIf { silent } else Recorded.UNSETTLED
        }
    }

    /** Once its end is forgotten, when it goes: by steps of six hours, so that its going dates the call no closer. */
    var goes: Long? = null
        private set

    val running: Boolean get() = end.at == null && !end.gone
    val noTime: Boolean get() = start.gone && end.gone
    val length: Long get() = (end.at?.elapsed ?: Long.MAX_VALUE) - (start.at?.elapsed ?: 0)

    /** When its last piece began, by the time since the phone started, for as long as a call may still begin beside that. */
    val lastBegan: Long? get() = parts.lastOrNull()?.asked?.elapsed

    /** Its last piece begins beside [call], which came after it. */
    fun begunBeside(call: Called) {
        parts.lastOrNull()?.let { if (it.call == null) it.call = call }
        namings.lastOrNull()?.takeIf { !it.beganInCall }?.beganIn(call)
        if (pieces == 1 && start.call == null && !start.gone) start.call = call
    }

    fun begunBeside(): Boolean = parts.lastOrNull()?.call != null

    fun endedBeside(call: Called) {
        if (end.call == null) end.call = call
        namings.lastOrNull()?.endedInCall = true
    }

    /** It runs in [call], now under [how]. */
    fun runs(call: Called, how: InCall) {
        calls[call] = calls[call].orEmpty() + how
        namings.lastOrNull()?.ranIn(call)
    }

    /** It ran on for [ms], outside any call or in one, with sound or [silenced]. */
    fun ran(ms: Long, call: Called?, how: InCall, silenced: Boolean) {
        if (call == null) outside = true else runs(call, how)
        if (silenced) silencedMs = silencedMs?.plus(ms) else heardMs = heardMs?.plus(ms)
    }

    /** Away from any call it was [silenced], or had sound, at [from]. */
    fun away(from: Long, silenced: Boolean) = (if (silenced) silent else heard).seen(from)

    /**
     * For [ms] more it ran as [how] says, a call's time ([inCall]) as what ran before it; with the screen [off] or on. A pause between two pieces
     * is no silence, but for the pause that a call's whole time counts as.
     */
    fun ranOn(ms: Long, how: Ran, off: Boolean, inCall: Boolean) {
        if (how.silenced && (inCall || !how.paused)) if (how.within) silencedAwayMs += ms else pausedSilencedMs += ms
        if (off) if (how.within) offMs = minOf(offMs + ms, RAN_ON_MS) else pausedOffMs = minOf(pausedOffMs + ms, RAN_ON_MS)
        forgetLength()
    }

    /** It goes on in no other: its last pause was none of its own. */
    fun ended() {
        pausedSilencedMs = 0
        pausedOffMs = 0
    }

    /** A call began, from [from] on. */
    fun callBegan(from: Long) {
        heard.callBegan(from)
        silent.callBegan(from)
    }

    /** No call that is still to come begins before [from]. */
    fun settledBy(from: Long) {
        heard.settledBy(from)
        silent.settledBy(from)
    }

    /** This one, which is over, and the [next], which it goes on in, as one: [next] may still run. */
    fun goesOnIn(next: HeldUse) = HeldUse(number, kind, source, camera, start, next.end, pieces?.let { count -> next.pieces?.plus(count) }, ArrayList(parts + next.parts), ArrayList(namings + next.namings)).also { both ->
        for (one in listOf(this, next)) for ((call, how) in one.calls) both.calls[call] = both.calls[call].orEmpty() + how
        both.outside = outside || next.outside
        both.heardMs = heardMs?.let { ms -> next.heardMs?.plus(ms) }
        both.silencedMs = silencedMs?.let { ms -> next.silencedMs?.plus(ms) }
        both.silencedAwayMs = silencedAwayMs + pausedSilencedMs + next.silencedAwayMs
        both.pausedSilencedMs = next.pausedSilencedMs
        both.dark = dark
        both.offMs = offMs + pausedOffMs + next.offMs
        both.pausedOffMs = next.pausedOffMs
        both.counted = counted || next.counted
        both.later = if (start.gone) later else next.later ?: later
        both.inLine = inLine || next.inLine
        both.heard = next.heard.after(heard)
        both.silent = next.silent.after(silent)
        both.away = Names(away).add(next.away)
        both.beside = if (beside == null && next.beside == null) null else Names(beside ?: Names()).add(next.beside ?: Names())
        both.shown = if (shown == null && next.shown == null) null else Names(shown ?: away).add(next.shown ?: next.away)
        both.goes = next.goes
        for (one in listOf(this, next)) {
            both.recordedOver.add(one.recordedOver)
        }
        both.callForgotten = callForgotten || next.callForgotten
        both.forgetPieces()
    }

    private fun forgetPieces() {
        if ((start.gone || end.gone) && pieces != 1) pieces = null
        forgetLength()
    }

    /** Of one that lost an edge only that it had silence is kept: for how long would tell where the edge was. */
    private fun forgetLength() {
        if (start.gone || end.gone) silencedAwayMs = minOf(silencedAwayMs, 1)
    }

    /** The questions it still waits for, of its pieces that are over and of the one that runs. */
    fun asked(): List<Asked> = parts.map { it.asked }

    /** Whether the apps of a piece are still to come. */
    val waits: Boolean get() = parts.any { it.asked.ranked.basis == Basis.NOT_YET }

    /** Nothing more comes for its pieces: those whose answer is whole need no question any more, nor the oldest of too many. */
    fun settle() {
        settledBy(Long.MAX_VALUE)
        val whole = parts.filterIndexed { i, part -> part.asked.open().isEmpty() && !part.late || parts.size - i > MOST_PARTS }
        whole.forEach(::take)
        parts.removeAll(whole.toSet())
        for (one in namings.filter { it.told }) {
            namings.remove(one)
            recordedOver.add(one)
        }
    }

    /** What Android's record tells of the whole of it, as far as its pieces are told; null where it was read for none. */
    val recorded: Recorded? get() = recorded { if (callForgotten) it.kept(start.gone || end.gone) else it.now() }

    private fun recorded(what: (Told) -> Recorded?): Recorded? {
        val told = Told().also { it.add(recordedOver) }
        namings.filterNot { it.waits }.forEach(told::add)
        // A name for the pieces before is not yet one for the whole.
        return what(told)?.let { if (recordWaits) it.and(Recorded.UNSETTLED) else it }
    }

    /** The one app that the record has for the whole of it, as if no call had been: what the history may name. [edge], where one of its edges is a call's there. */
    fun recordedAlone(edge: Boolean): String? = recorded { it.kept(edge) }?.takeIf { it.answer == Recorded.Answer.ONE }?.apps?.single()

    /** Of one that lost an edge to a call, where Android's record has one app: it stands alone, in place of all that were active then. */
    val alone: String? get() = if (start.gone || end.gone) recordedAlone(edge = true) else null

    /** Whether the record may still name the app: it runs, or is just over. */
    val recordWaits: Boolean get() = namings.any { it.waits }

    /** The apps of [part] are told, for good. */
    private fun take(part: Part) {
        val asked = part.asked
        if (shown == null && (part.call != null || asked.first !== asked.away)) shown = Names(away)
        shown?.add(asked.shown)
        if (part.call == null) away.add(asked.kept) else beside = (beside ?: Names()).add(undated(asked.kept))
    }

    /** Forgets each call that is [over]; the log began, or was cleared, at [since], and [another] gives a number that says no place. Whether anything went. */
    fun forget(since: Long, another: () -> Long, over: (Called) -> Boolean): Boolean {
        val touched = calls.keys.any(over) || listOf(start.call, end.call).any { it != null && over(it) } || parts.any { it.call?.let(over) == true }
        if (!touched) return false
        callForgotten = true
        calls.keys.removeAll(over)
        heardMs = null
        silencedMs = null
        parts.forEach { it.asked.forgetCall() }
        for (part in parts.filter { it.call?.let(over) == true }) {
            part.late = part.asked.ranked.basis == Basis.NOT_YET
            if (part.late) continue
            take(part)
            part.asked.forgetMoments()
            parts.remove(part)
        }
        val ended = end.at?.elapsed
        if (start.call?.let(over) == true) later = start.at?.let { step(it.elapsed, since) + WIDE_MS }
        if (start.forget(over)) number = another()
        if (end.forget(over) && ended != null) goes = goesAt(ended, start.at?.elapsed ?: since)
        forgetPieces()
        // As the history has it: with both its times, of the pieces begun away from any call alone; else of all of them.
        shown = Names(away).also { if (start.gone || end.gone) it.add(beside ?: Names()) }
        return true
    }

    /**
     * Whether both its edges are its own as far as is known, a call that is still to come beginning at [open] at the earliest: where it began
     * just before that, the beginning may yet be the call's; where it ended just before, it counts as one that runs, in a call too, since
     * another piece may yet go on from it.
     */
    fun own(open: Long): Boolean {
        val began = start.at?.takeIf { start.call == null } ?: return false
        return !SensorLog.near(began.elapsed, open) && ownEnd(open)
    }

    private fun ownEnd(open: Long) = SensorLog.near(end.at?.elapsed, open) || end.call == null && !end.gone

    /** Whether one that a call began, and that the line has by now, goes on to count in it: until its own end, or a call's. */
    fun staysInLine(open: Long): Boolean = inLine && ownEnd(open)

    /**
     * Whether one that a call began stands in the line from an unlock at [now] on, the screen having gone off at [off] first since the last: once the
     * step after the call's own next one is over, six to twelve hours after it began, and only where it still ran then. So a recorder cannot stay out
     * of the line by beginning in a call, or under a mode that looks like one as the log begins. That it is there, and that it was not before, tell the
     * call no closer than to six hours, as in the number ([countsFrom]); by its own six hours they would tell it as close as two unlocks lie.
     */
    fun entersLine(now: Long, off: Long, since: Long, open: Long): Boolean {
        val from = (if (start.gone) later else start.at?.takeIf { start.call != null }?.let { step(it.elapsed, since) + WIDE_MS }) ?: return false
        val until = end.at?.elapsed ?: now
        return !inLine && until >= maxOf(from, off) && ownEnd(open) && !besideCall(now) && whileOff()
    }

    /** Whether it had sound away from any call, as its card says; a camera has. */
    val sounded: Boolean get() = kind == SensorKind.CAMERA || heard.held

    /** It lost its beginning, and is not in the line: for how long it ran is held nowhere. */
    val lengthUntold: Boolean get() = start.gone && !inLine

    /**
     * Whether it counts as a use while the screen was off, [more] milliseconds of it not told yet: it began so, or ran on for [RAN_ON_MS]. So
     * a camera that is closed as the phone is locked is none, nor one that opens as the screen comes on.
     */
    fun whileOff(more: Long = 0): Boolean = dark || offMs + more >= RAN_ON_MS

    /** Whether some moment lies in it and in [other]. */
    fun meets(other: HeldUse): Boolean {
        fun begins(one: HeldUse) = one.start.at?.elapsed ?: Long.MIN_VALUE
        fun ends(one: HeldUse) = one.end.at?.elapsed ?: Long.MAX_VALUE
        return begins(this) <= ends(other) && begins(other) <= ends(this)
    }

    /**
     * From when on a use counts that a call began or cut, by steps of six hours from [since], when the log began or was cleared; null where
     * both its edges are its own, or both a call's. **When it counts, and that it did not before, must tell the call no closer than its card
     * does** (ADR 0060, decision 3, amended 2026-12-25). So it goes by what the card tells in any case, never by when the call was:
     * - one that a call cut, by the first unlock that passed it over ([passedOver]): the step after that;
     * - one that a call began, by its own end: the step after that. While it runs it has none, and the step after the call's own next one takes
     *   its place: with that next one alone, one that ended just after a step, not counted at it, would have begun just before its end.
     */
    fun countsFrom(since: Long): Long? {
        val (began, ended) = (start.gone || start.call != null) to (end.gone || end.call != null)
        if (began == ended) return null
        if (ended) return later
        end.at?.let { return step(it.elapsed, since) }
        return start.at?.let { step(it.elapsed, since) + WIDE_MS } ?: later
    }

    /** An unlock at [at] did not count it. */
    fun passedOver(at: Long, since: Long) {
        if (end.gone || end.call != null) later = later ?: step(at, since)
    }

    /** Whether it still runs in its call at [now], or just after it. */
    fun besideCall(now: Long): Boolean = start.call?.touches(now, SensorLog.NEAR_CALL_MS) == true

    val inferred: Inferred
        get() = parts.fold(Names(shown ?: away)) { names, part -> names.add(part.asked.shown) }.inferred().let { names -> alone?.let { undated(names.only(it)) } ?: names }

    /** Its apps where it has no time at all: of none is told that it was active then. */
    val undated: Inferred
        get() = parts.fold(Names(away).add(beside ?: Names())) { names, part -> names.add(part.asked.kept) }.inferred().let { names -> undated(alone?.let(names::only) ?: names) }

    val during: SeenUse.During
        get() = when {
            calls.isEmpty() -> SeenUse.During.NO
            calls.values.none { InCall.YES in it } -> SeenUse.During.MAYBE
            outside || calls.values.any { InCall.MAYBE in it } -> SeenUse.During.PARTLY
            else -> SeenUse.During.THROUGHOUT
        }

    /** The recording's silence; once a call it ran in is forgotten, that away from the calls. */
    fun silence(silencedNow: Boolean): SensorUse.Silence? {
        if (kind == SensorKind.CAMERA) return null
        val (sound, silence) = heardMs to silencedMs
        val (some, all) = when {
            sound == null || silence == null -> (silent.held && (silencedAwayMs > 0 || !heard.held)) to !heard.held
            sound + silence == 0L -> silencedNow to true
            else -> (silence > 0) to (sound == 0L)
        }
        return if (!some) SensorUse.Silence.NEVER else if (all) SensorUse.Silence.THROUGHOUT else SensorUse.Silence.PARTLY
    }

    /** How long it had silence; not of one that lost an edge, which was as long at the least. */
    val silenceMs: Long? get() = (silencedMs ?: silencedAwayMs).takeIf { kind == SensorKind.MICROPHONE && !start.gone && !end.gone }

    companion object {
        /** The most questions held of one use's pieces that no reading has answered, as without usage access. */
        const val MOST_PARTS = 32

        /** How wide a stretch a call must be able to lie in, for a word that there was one ([SensorHistory.ENOUGH_MS] likewise). */
        const val WIDE_MS = SensorHistory.ENOUGH_MS

        /** How long one that began with the screen on runs on with it off to count as a use of that time. A choice, not a measurement. */
        const val RAN_ON_MS = 10_000L

        /** How long after its end a use is held. */
        const val DAY_MS = 24 * 3_600_000L

        /** The next step of six hours from [since] on after [at]. */
        fun step(at: Long, since: Long): Long = since + ((at - since).coerceAtLeast(0) / WIDE_MS + 1) * WIDE_MS

        /** When one goes whose end, at [ended], is a call's: a day after the last step of six hours from [from] before it. */
        fun goesAt(ended: Long, from: Long): Long = from + (ended - from).coerceAtLeast(0) / WIDE_MS * WIDE_MS + DAY_MS

        /** The apps with no reason that says when, as the day's record of the history has them ([Reason.AT_ANY_TIME]). */
        fun undated(names: Inferred): Inferred = when (names.basis) {
            Basis.EVENTS -> names.copy(candidates = names.candidates.map { it.copy(reasons = it.reasons intersect Reason.AT_ANY_TIME) })
            Basis.NOT_YET, Basis.NO_ACCESS -> names
            else -> Inferred(Basis.NOT_TOLD)
        }
    }
}
