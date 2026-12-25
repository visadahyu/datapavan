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
    /** Its early end ([PhoneCall.overBy]), the next normal mode, and when the mode stopped being the phone's own, by the time since the phone started. */
    var early: Long? = null
    var ended: Long? = null
    var left: Long? = null

    /** From when on no edge is its, though no normal mode came. */
    val limit: Long? get() = early?.plus(LATE_MS)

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

    constructor(number: Long, kind: SensorKind, source: Int?, camera: String?, at: Moment, by: Edge, call: Called?, asked: Asked) :
        this(number, kind, source, camera, End(at, by, call), End(), 1, arrayListOf(Part(asked, call)))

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
     * What is told in their place then: how long it had silence away from any call, as is told of a use that no call lay in, or its lack
     * would tell of one; and whether it had sound at all, or one that had it in the call alone would be said to have none.
     */
    private var silencedAwayMs = 0L
    private var sounded = false
    private var heard = Away()
    private var silent = Away()

    /**
     * The apps of the pieces whose answer is whole: of those begun away from any call, as the history would tell them; of the
     * others, with no reason that says when; and as "Now" shows them, where that is not the first of these alone.
     */
    private var away = Names()
    private var beside: Names? = null
    private var shown: Names? = null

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
        if (pieces == 1 && start.call == null && !start.gone) start.call = call
    }

    fun begunBeside(): Boolean = parts.lastOrNull()?.call != null

    fun endedBeside(call: Called) {
        if (end.call == null) end.call = call
    }

    /** It runs in [call], now under [how]. */
    fun runs(call: Called, how: InCall) {
        calls[call] = calls[call].orEmpty() + how
    }

    /** It ran on for [ms], outside any call or in one, with sound or [silenced]. */
    fun ran(ms: Long, call: Called?, how: InCall, silenced: Boolean) {
        if (call == null) outside = true else runs(call, how)
        if (silenced) silencedMs = silencedMs?.plus(ms) else heardMs = heardMs?.plus(ms)
        if (!silenced) sounded = true
    }

    /** Away from any call it was [silenced], or had sound, from [from] to [until]. */
    fun away(from: Long, until: Long, silenced: Boolean) {
        (if (silenced) silent else heard).seen(from)
        if (silenced) silencedAwayMs += until - from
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
    fun goesOnIn(next: HeldUse) = HeldUse(number, kind, source, camera, start, next.end, pieces?.let { count -> next.pieces?.plus(count) }, ArrayList(parts + next.parts)).also { both ->
        both.forgetPieces()
        for (one in listOf(this, next)) for ((call, how) in one.calls) both.calls[call] = both.calls[call].orEmpty() + how
        both.outside = outside || next.outside
        both.heardMs = heardMs?.let { ms -> next.heardMs?.plus(ms) }
        both.silencedMs = silencedMs?.let { ms -> next.silencedMs?.plus(ms) }
        both.silencedAwayMs = silencedAwayMs + next.silencedAwayMs
        both.sounded = sounded || next.sounded
        both.heard = next.heard.after(heard)
        both.silent = next.silent.after(silent)
        both.away = Names(away).add(next.away)
        both.beside = if (beside == null && next.beside == null) null else Names(beside ?: Names()).add(next.beside ?: Names())
        both.shown = if (shown == null && next.shown == null) null else Names(shown ?: away).add(next.shown ?: next.away)
        both.goes = next.goes
    }

    private fun forgetPieces() {
        if ((start.gone || end.gone) && pieces != 1) pieces = null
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
    }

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
        if (start.forget(over)) number = another()
        if (end.forget(over) && ended != null) goes = goesAt(ended, start.at?.elapsed ?: since)
        forgetPieces()
        // As the history has it: with both its times, of the pieces begun away from any call alone; else of all of them.
        shown = Names(away).also { if (start.gone || end.gone) it.add(beside ?: Names()) }
        return true
    }

    val inferred: Inferred
        get() = parts.fold(Names(shown ?: away)) { names, part -> names.add(part.asked.shown) }.inferred()

    /** Its apps where it has no time at all: of none is told that it was active then. */
    val undated: Inferred
        get() = parts.fold(Names(away).add(beside ?: Names())) { names, part -> names.add(part.asked.kept) }.inferred().let(::undated)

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
            sound == null || silence == null -> (silent.held && (silencedAwayMs > 0 || !sounded)) to (!heard.held && !sounded)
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

        /** How long after its end a use is held. */
        const val DAY_MS = 24 * 3_600_000L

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
